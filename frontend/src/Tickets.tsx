import React, { useState, useEffect, useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from './AuthContext';
import { useSearchParams } from 'react-router-dom';
import { prepareImage } from './imageUtils';
import { AuthImageButton } from './authFiles';
import type { Ticket, TicketStatus } from './types';

const API = import.meta.env.VITE_API_URL || '';

const LANGUAGES = [
  { code: 'en', label: 'EN' },
  { code: 'de', label: 'DE' },
  { code: 'it', label: 'IT' },
  { code: 'fr', label: 'FR' },
  { code: 'ro', label: 'RO' }
];

function LanguageSwitcher() {
  const { i18n } = useTranslation();
  return (
    <div className="lang-switcher">
      {LANGUAGES.map(l => (
        <button
          key={l.code}
          className={`lang-btn${i18n.language === l.code ? ' active' : ''}`}
          onClick={() => i18n.changeLanguage(l.code)}
        >
          {l.label}
        </button>
      ))}
    </div>
  );
}

function Tickets() {
  const { t } = useTranslation();
  const { user, authHeader, fetchUnreadCount } = useAuth();
  const [searchParams] = useSearchParams();
  const filterApartmentId = searchParams.get('apartmentId');
  const [tickets, setTickets] = useState<Ticket[]>([]);
  const [loading, setLoading] = useState(true);
  const [showForm, setShowForm] = useState(false);
  const [form, setForm] = useState({ title: '', description: '' });
  const [selectedFiles, setSelectedFiles] = useState<File[]>([]);
  const fileInputRef = useRef<HTMLInputElement>(null);
  const isAdminOrOwner = user?.role === 'OWNER' || user?.role === 'ADMIN';
  const isTenant = user?.role === 'TENANT';

  useEffect(() => {
    fetchTickets();
  }, []);

  const fetchTickets = async () => {
    setLoading(true);
    let url;
    if (filterApartmentId) {
      url = `${API}/api/apartments/${filterApartmentId}/tickets`;
    } else if (isAdminOrOwner) {
      url = `${API}/api/tickets`;
    } else {
      url = `${API}/api/apartments/${user?.apartmentId}/tickets`;
    }

    const res = await fetch(url, { headers: authHeader() });
    if (res.ok) {
      const data = await res.json();
      setTickets(data);
    }
    setLoading(false);
    if (isAdminOrOwner) fetchUnreadCount();
  };

  const handleCreateTicket = async (e: React.FormEvent<HTMLFormElement>) => {
    e.preventDefault();

    const res = await fetch(`${API}/api/apartments/${user?.apartmentId}/tickets`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', ...authHeader() },
      body: JSON.stringify(form)
    });

    if (res.ok) {
      const ticket: Ticket = await res.json();

      for (const file of selectedFiles) {
        const formData = new FormData();
        let prepared;
        try {
          prepared = await prepareImage(file);
        } catch (err) {
          continue;
        }
        formData.append('file', prepared);
        await fetch(`${API}/api/tickets/${ticket.id}/photos`, {
          method: 'POST',
          headers: authHeader(),
          body: formData
        });
      }
    }

    setForm({ title: '', description: '' });
    setSelectedFiles([]);
    setShowForm(false);
    fetchTickets();
  };

  const handlePhotoUpload = async (ticketId: number, file: File | undefined) => {
    if (!file) return;
    const formData = new FormData();
    let prepared;
    try {
      prepared = await prepareImage(file);
    } catch (err) {
      alert(t('apartmentList.photoUploadError'));
      return;
    }
    formData.append('file', prepared);
    const res = await fetch(`${API}/api/tickets/${ticketId}/photos`, {
      method: 'POST',
      headers: authHeader(),
      body: formData
    });
    if (res.ok) {
      fetchTickets();
    } else if (res.status === 400) {
      alert(t('inputRefused'));
    }
  };

  const handleStatusChange = async (ticketId: number, newStatus: TicketStatus) => {
    await fetch(`${API}/api/tickets/${ticketId}`, {
      method: 'PATCH',
      headers: { 'Content-Type': 'application/json', ...authHeader() },
      body: JSON.stringify({ status: newStatus })
    });
    fetchTickets();
  };

  const canAddPhoto = (ticket: Ticket) => {
    if (isAdminOrOwner) return true;
    if (isTenant && ticket.createdBy && ticket.createdBy.id === user?.id) return true;
    return false;
  };

  const statusColor = (status: TicketStatus) => {
    switch (status) {
      case 'NEW': return '#3b82f6';
      case 'IN_PROGRESS': return '#f59e0b';
      case 'DONE': return '#22c55e';
      case 'REJECTED': return '#ef4444';
      default: return '#6b7280';
    }
  };

  const statusLabel = (status: TicketStatus) => {
    switch (status) {
      case 'NEW': return t('tickets.status.NEW');
      case 'IN_PROGRESS': return t('tickets.status.IN_PROGRESS');
      case 'DONE': return t('tickets.status.DONE');
      case 'REJECTED': return t('tickets.status.REJECTED');
      default: return status;
    }
  };

  if (loading) {
    return (
      <div className="app">
        <header>
          <h1>{t('tickets.title')}{filterApartmentId ? ` — ${t('tickets.apartmentLabel')} ${filterApartmentId}` : ''}</h1>
          <div className="header-right">
            {filterApartmentId ? <a href={`/apartments/${filterApartmentId}`} className="btn-back">{t('tickets.backToApartment')}</a> : <a href="/" className="btn-back">{t('back')}</a>}
          </div>
        </header>
        <p className="empty">{t('loading')}</p>
      </div>
    );
  }

  return (
    <div className="app">
      <header>
        <h1>{t('tickets.title')}{filterApartmentId ? ` — ${t('tickets.apartmentLabel')} ${filterApartmentId}` : ''}</h1>
        <div className="header-right">
          <span className="header-user">{user?.username} ({user?.role})</span>
          <LanguageSwitcher />
          {isTenant && user?.apartmentId && (
            <button className="btn-primary" onClick={() => setShowForm(!showForm)}>
              {showForm ? t('cancel') : t('tickets.newTicket')}
            </button>
          )}
          {filterApartmentId ? <a href={`/apartments/${filterApartmentId}`} className="btn-back">{t('tickets.backToApartment')}</a> : <a href="/" className="btn-back">{t('back')}</a>}
        </div>
      </header>

      {showForm && isTenant && (
        <form className="apartment-form" onSubmit={handleCreateTicket}>
          <input
            name="title"
            placeholder={t('tickets.ticketTitle')}
            value={form.title}
            onChange={(e) => setForm({ ...form, title: e.target.value })}
            required
          />
          <textarea
            name="description"
            placeholder={t('tickets.describeIssue')}
            value={form.description}
            onChange={(e) => setForm({ ...form, description: e.target.value })}
          />
          <div className="ticket-photo-upload">
            <label className="btn-upload large">
              {selectedFiles.length > 0 ? t('tickets.photosSelected', { count: selectedFiles.length }) : t('tickets.addPhotos')}
              <input
                type="file"
                accept="image/*"
                multiple
                hidden
                ref={fileInputRef}
                onChange={(e) => {
                  const remaining = 5 - selectedFiles.length;
                  const newFiles = Array.from(e.target.files ?? []).slice(0, remaining);
                  setSelectedFiles([...selectedFiles, ...newFiles]);
                }}
              />
            </label>
            {selectedFiles.length > 0 && (
              <div className="selected-previews">
                {selectedFiles.map((f, i) => (
                  <div key={i} className="selected-preview-item">
                    <img src={URL.createObjectURL(f)} alt={f.name} className="selected-preview-thumb" />
                    <button type="button" className="btn-remove-photo" onClick={() => {
                      setSelectedFiles(selectedFiles.filter((_, idx) => idx !== i));
                    }}>×</button>
                  </div>
                ))}
              </div>
            )}
          </div>
          <button type="submit" className="btn-primary">{t('tickets.submitTicket')}</button>
        </form>
      )}

      {tickets.length === 0 ? (
        <p className="empty">{t('tickets.noTickets')}</p>
      ) : (
        <div className="ticket-list">
          {tickets.map(ticket => (
            <div key={ticket.id} className="ticket-card">
              <div className="ticket-header">
                <h3>{isAdminOrOwner && ticket.apartment ? `[${ticket.apartment.title}] ${ticket.title}` : ticket.title}</h3>
                <span
                  className="ticket-status"
                  style={{ backgroundColor: statusColor(ticket.status) }}
                >
                  {statusLabel(ticket.status)}
                </span>
              </div>
              {ticket.description && (
                <p className="ticket-description">{ticket.description}</p>
              )}
              {ticket.photoPaths && ticket.photoPaths.length > 0 && (
                <div className="ticket-photos">
                  {ticket.photoPaths.map((photo, i) => (
                    <AuthImageButton
                      key={i}
                      src={`${API}/api/tickets/photos/${photo}`}
                      headers={authHeader()}
                      alt={`Photo ${i + 1}`}
                      className="ticket-photo-thumb"
                      buttonClassName="ticket-photo-button"
                    />
                  ))}
                </div>
              )}
              <div className="ticket-meta">
                {ticket.apartment && (
                  <span className="ticket-apartment">
                    {t('tickets.apt')} {ticket.apartment.title}
                  </span>
                )}
                {ticket.createdBy && (
                  <span className="ticket-author">
                    {t('tickets.by')} {ticket.createdBy.username}
                  </span>
                )}
                <span className="ticket-date">
                  {new Date(ticket.createdAt).toLocaleDateString()}
                </span>
              </div>
              <div className="ticket-actions-row">
                {canAddPhoto(ticket) && (!ticket.photoPaths || ticket.photoPaths.length < 5) && (
                  <label className="btn-upload btn-sm">
                    {t('tickets.addPhoto')}
                    <input
                      type="file"
                      accept="image/*"
                      hidden
                      onChange={(e) => handlePhotoUpload(ticket.id, e.target.files?.[0])}
                    />
                  </label>
                )}
                {isAdminOrOwner && (
                  <div className="ticket-actions">
                    {ticket.status !== 'NEW' && (
                      <button
                        className="btn-sm"
                        onClick={() => handleStatusChange(ticket.id, 'NEW')}
                      >
                        {t('tickets.status.NEW')}
                      </button>
                    )}
                    {ticket.status !== 'IN_PROGRESS' && (
                      <button
                        className="btn-sm btn-warning"
                        onClick={() => handleStatusChange(ticket.id, 'IN_PROGRESS')}
                      >
                        {t('tickets.status.IN_PROGRESS')}
                      </button>
                    )}
                    {ticket.status !== 'DONE' && (
                      <button
                        className="btn-sm btn-success"
                        onClick={() => handleStatusChange(ticket.id, 'DONE')}
                      >
                        {t('tickets.status.DONE')}
                      </button>
                    )}
                    {ticket.status !== 'REJECTED' && (
                      <button
                        className="btn-sm btn-danger"
                        onClick={() => handleStatusChange(ticket.id, 'REJECTED')}
                      >
                        {t('tickets.status.REJECTED')}
                      </button>
                    )}
                  </div>
                )}
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

export default Tickets;
