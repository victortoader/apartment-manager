import React, { useState, useEffect } from 'react';
import { useParams, Link } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from './AuthContext';
import { applicationFields, applicationSections } from './vocabulary';

const API = process.env.REACT_APP_API_URL || '';

const SECTIONS = applicationSections.map(({ key }) => ({ key, labelKey: `application.section.${key}` }));

// stored field name -> translation key, and the stored names of each section, in the order of the form
const FORM_LABELS = Object.fromEntries(applicationFields.map((field) => [field.name, `application.${field.messageKey}`]));
const FIELD_NAMES_BY_SECTION = Object.fromEntries(applicationSections.map(({ key }) =>
  [key, applicationFields.filter((field) => field.section === key).map((field) => field.name)]));

function ApartmentApplications() {
  const { t } = useTranslation();
  const { id } = useParams();
  const { authHeader } = useAuth();
  const [applications, setApplications] = useState([]);
  const [apartment, setApartment] = useState(null);
  const [loading, setLoading] = useState(true);
  const [expandedApp, setExpandedApp] = useState(null);

  const downloadFile = async (fileName, originalName) => {
    const res = await fetch(`${API}/api/applications/files/${fileName}`, { headers: authHeader() });
    if (!res.ok) return;
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = originalName;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    URL.revokeObjectURL(url);
  };

  useEffect(() => {
    Promise.all([
      fetch(`${API}/api/apartments/${id}`, { headers: authHeader() }).then(r => r.ok ? r.json() : null),
      fetch(`${API}/api/applications?apartmentId=${id}`, { headers: authHeader() }).then(r => r.ok ? r.json() : [])
    ]).then(([apt, apps]) => {
      setApartment(apt);
      setApplications(apps);
      setLoading(false);
    });
  }, [id]);

  const parseFormData = (app) => {
    if (!app.formData) return null;
    try { return JSON.parse(app.formData); } catch { return null; }
  };

  if (loading) return <div className="app"><p>{t('loading')}</p></div>;

  return (
    <div className="app">
      <header>
        <Link to="/" className="btn-back">{t('detail.back')}</Link>
        <h1>{apartment ? apartment.title : t('loading')} — {t('detail.applications')}</h1>
      </header>

      <div className="application-page-list">
        {applications.length === 0 ? (
          <p className="empty-protocols">{t('apartmentList.noApplications')}</p>
        ) : (
          applications.map(app => {
            const formData = parseFormData(app);
            const isExpanded = expandedApp === app.id;
            return (
              <div key={app.id} className="application-page-card">
                <div className="application-page-header" onClick={() => setExpandedApp(isExpanded ? null : app.id)}>
                  <div className="application-page-summary">
                    <span className="application-page-name">{app.applicantName}</span>
                    <span className="application-page-date">{new Date(app.submittedAt).toLocaleDateString()}</span>
                  </div>
                  <div className="application-page-actions">
                    {app.storedFileName.split(', ').map((fn, i) => (
                      <button key={i} className="btn-sm" onClick={e => { e.stopPropagation(); downloadFile(fn, (app.originalFileName.split(', ')[i]) || fn); }}>
                        {(app.originalFileName.split(', ')[i]) || fn}
                      </button>
                    ))}
                    <span className="apply-section-arrow">{isExpanded ? '▾' : '▸'}</span>
                  </div>
                </div>
                {isExpanded && formData && (
                  <div className="application-page-body">
                    {SECTIONS.map(section => {
                      const fieldNames = FIELD_NAMES_BY_SECTION[section.key] || [];
                      const hasData = fieldNames.some(n => formData[n] && formData[n].trim());
                      if (!hasData) return null;
                      return (
                        <div key={section.key} className="application-page-section">
                          <h4>{t(section.labelKey)}</h4>
                          <table className="application-page-table">
                            <tbody>
                              {fieldNames.map(name => {
                                const val = formData[name];
                                if (!val || !val.trim()) return null;
                                return (
                                  <tr key={name}>
                                    <td className="app-table-label">{t(FORM_LABELS[name] || name)}</td>
                                    <td className="app-table-value">{val}</td>
                                  </tr>
                                );
                              })}
                            </tbody>
                          </table>
                        </div>
                      );
                    })}
                  </div>
                )}
                {isExpanded && !formData && (
                  <div className="application-page-body">
                    <p className="empty-protocols">{t('application.noFormData')}</p>
                  </div>
                )}
              </div>
            );
          })
        )}
      </div>
    </div>
  );
}

export default ApartmentApplications;
