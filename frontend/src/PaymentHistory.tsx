import React, { useState, useEffect } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import { useTranslation } from 'react-i18next';
import { useAuth } from './AuthContext';
import ApartmentHeader from './ApartmentHeader';
import PaidBills from './PaidBills';
import type { Apartment } from './types';

const API = import.meta.env.VITE_API_URL || '';

// Every month of bills and proofs of payment of one apartment. The apartment page shows only the latest month.
function PaymentHistory() {
  const { t } = useTranslation();
  const { id } = useParams();
  const navigate = useNavigate();
  const { authHeader } = useAuth();
  const [apartment, setApartment] = useState<Apartment | null>(null);

  useEffect(() => {
    const load = async () => {
      const res = await fetch(`${API}/api/apartments/${id}`, { headers: authHeader() });
      if (res.ok) {
        setApartment(await res.json());
      } else if (res.status === 403 || res.status === 404 || res.status === 500) {
        navigate('/'); // a denied tenant gets 500 here (see backend/AGENTS.md)
      }
    };
    load();
  }, [id]);

  if (!apartment) return <div className="app"><p>{t('loading')}</p></div>;

  return (
    <div className="app">
      <ApartmentHeader apartment={apartment} backTo={`/apartments/${id}`} />
      <div className="payment-history">
        <PaidBills apartmentId={id as string} showAll />
      </div>
    </div>
  );
}

export default PaymentHistory;
